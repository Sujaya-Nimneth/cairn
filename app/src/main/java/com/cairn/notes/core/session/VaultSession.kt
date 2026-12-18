package com.cairn.notes.core.session

import android.os.SystemClock
import android.security.keystore.KeyPermanentlyInvalidatedException
import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.VaultCrypto
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.data.local.VaultDatabaseProvider
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.model.VaultMetadataLoadResult
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide vault state machine. Owns the only path that opens the
 * SQLCipher database and the only path that clears key material.
 *
 * All mutable fields and every [LockState] transition are guarded by
 * [stateLock]. [lock] flips the state synchronously so the unlocked UI
 * unmounts immediately, then closes the database and clears the key on
 * [Dispatchers.IO]. [transitionMutex] serializes create/unlock/wipe, and
 * [epoch] lets an unlock that overlapped a lock abort instead of publishing
 * an unlocked state after the vault was torn down.
 */
@Singleton
class VaultSession @Inject constructor(
    private val metadataStore: VaultMetadataStore,
    private val settingsRepository: SettingsRepository,
    private val databaseProvider: VaultDatabaseProvider,
    private val keyStore: VaultKeyStore,
    private val biometricVaultKey: BiometricVaultKey,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<LockState>(LockState.Initializing)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val stateLock = Any()
    private val transitionMutex = Mutex()

    @Volatile
    private var currentSettings = AppSettings()

    private var autoLockJob: Job? = null
    private var backgroundedAt: Long? = null
    private var lastMetadata: VaultMetadata? = null
    private var biometricMetadata: BiometricMetadata? = null
    private var pendingBiometricAlias: String? = null

    private var externalFlowDepth = 0
    private var externalFlowTimeoutJob: Job? = null

    /** Non-null while the database is closing and the key store is clearing. */
    private var teardown: CompletableDeferred<Unit>? = null

    /** Incremented on every lock/wipe so an in-flight unlock can abort. */
    private var epoch = 0L

    init {
        scope.launch {
            settingsRepository.settings
                .catch { emit(AppSettings()) }
                .collect { currentSettings = it }
        }
    }

    suspend fun initialize() {
        transitionMutex.withLock {
            synchronized(stateLock) {
                if (_state.value != LockState.Initializing) return
            }
            initializeLocked()
        }
    }

    suspend fun retryInitialize() {
        transitionMutex.withLock {
            val canRetry = synchronized(stateLock) {
                _state.value is LockState.StorageError || _state.value == LockState.Initializing
            }
            if (!canRetry) return
            synchronized(stateLock) {
                _state.value = LockState.Initializing
            }
            initializeLocked()
        }
    }

    private suspend fun initializeLocked() {
        val metadataState = metadataStore.loadVaultMetadataState()
        val hasDb = try {
            withContext(Dispatchers.IO) { databaseProvider.hasDatabaseFiles() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            synchronized(stateLock) {
                lastMetadata = null
                biometricMetadata = null
                _state.value = LockState.StorageError(VaultStorageError.UNREADABLE_STORAGE)
            }
            return
        }

        when (metadataState) {
            is VaultMetadataLoadResult.Valid -> {
                val storedBiometric = try {
                    metadataStore.loadBiometricMetadata()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    null
                }
                val validBiometric = storedBiometric?.takeIf { biometricVaultKey.hasKey(it.alias) }
                if (storedBiometric != null && validBiometric == null) {
                    try {
                        metadataStore.clearBiometricMetadata()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Best-effort cleanup of stale biometric metadata.
                    }
                }
                synchronized(stateLock) {
                    lastMetadata = metadataState.metadata
                    biometricMetadata = validBiometric
                    _state.value = LockState.Locked
                }
            }
            VaultMetadataLoadResult.Missing -> {
                synchronized(stateLock) {
                    lastMetadata = null
                    biometricMetadata = null
                    _state.value = if (hasDb) {
                        LockState.StorageError(VaultStorageError.DATABASE_WITHOUT_METADATA)
                    } else {
                        LockState.NoVault
                    }
                }
            }
            is VaultMetadataLoadResult.Incomplete -> {
                synchronized(stateLock) {
                    lastMetadata = null
                    biometricMetadata = null
                    _state.value = LockState.StorageError(VaultStorageError.CORRUPTED_METADATA)
                }
            }
            is VaultMetadataLoadResult.Unreadable -> {
                synchronized(stateLock) {
                    lastMetadata = null
                    biometricMetadata = null
                    _state.value = LockState.StorageError(VaultStorageError.UNREADABLE_STORAGE)
                }
            }
        }
    }

    suspend fun createVault(passphrase: CharArray): VaultOutcome =
        withContext(Dispatchers.Default) {
            try {
                transitionMutex.withLock {
                    val startEpoch = synchronized(stateLock) {
                        if (_state.value != LockState.NoVault) {
                            return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                        }
                        epoch
                    }
                    if (passphrase.size < VaultCrypto.MIN_PASSPHRASE_LENGTH) {
                        return@withLock VaultOutcome.Failure(VaultError.WEAK_PASSPHRASE)
                    }

                    val currentMetadataState = metadataStore.loadVaultMetadataState()
                    val hasDb = try {
                        withContext(Dispatchers.IO) { databaseProvider.hasDatabaseFiles() }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        synchronized(stateLock) {
                            _state.value = LockState.StorageError(VaultStorageError.UNREADABLE_STORAGE)
                        }
                        return@withLock VaultOutcome.Failure(VaultError.STORAGE)
                    }
                    if (currentMetadataState !is VaultMetadataLoadResult.Missing || hasDb) {
                        initializeLocked()
                        return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }

                    val created = try {
                        VaultCrypto.create(passphrase)
                    } catch (error: IllegalArgumentException) {
                        return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }
                    try {
                        val written = try {
                            metadataStore.saveVaultMetadataIfAbsent(created.metadata)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            return@withLock VaultOutcome.Failure(VaultError.STORAGE)
                        }
                        if (!written) {
                            initializeLocked()
                            return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                        }
                        synchronized(stateLock) {
                            lastMetadata = created.metadata
                            biometricMetadata = null
                        }
                        try {
                            if (openAndInstall(created.dek, startEpoch)) {
                                VaultOutcome.Success
                            } else {
                                synchronized(stateLock) {
                                    _state.value = LockState.Locked
                                }
                                VaultOutcome.Failure(VaultError.LOCKED)
                            }
                        } catch (cancelled: CancellationException) {
                            synchronized(stateLock) {
                                if (_state.value == LockState.NoVault) {
                                    _state.value = LockState.Locked
                                }
                            }
                            throw cancelled
                        } catch (error: Throwable) {
                            val dbCreated = runCatching {
                                withContext(NonCancellable + Dispatchers.IO) {
                                    databaseProvider.hasDatabaseFiles()
                                }
                            }.getOrDefault(true)
                            val rolledBack = if (!dbCreated) {
                                runCatching {
                                    withContext(NonCancellable) {
                                        metadataStore.clearVaultMetadataIfMatches(created.metadata)
                                    }
                                }.getOrDefault(false)
                            } else {
                                false
                            }
                            synchronized(stateLock) {
                                if (rolledBack) {
                                    lastMetadata = null
                                    _state.value = LockState.NoVault
                                } else {
                                    _state.value = LockState.Locked
                                }
                            }
                            VaultOutcome.Failure(VaultError.STORAGE)
                        }
                    } finally {
                        created.dek.fill(0)
                    }
                }
            } finally {
                passphrase.fill('\u0000')
            }
        }

    suspend fun unlock(passphrase: CharArray): VaultOutcome =
        withContext(Dispatchers.Default) {
            try {
                transitionMutex.withLock {
                    val startEpoch = synchronized(stateLock) {
                        if (_state.value == LockState.Unlocked) {
                            return@withLock VaultOutcome.Success
                        }
                        if (_state.value != LockState.Locked) {
                            return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                        }
                        epoch
                    }
                    val metadata = synchronized(stateLock) { lastMetadata }
                        ?: when (val loaded = metadataStore.loadVaultMetadataState()) {
                            is VaultMetadataLoadResult.Valid -> loaded.metadata
                            is VaultMetadataLoadResult.Unreadable -> {
                                return@withLock VaultOutcome.Failure(VaultError.STORAGE)
                            }
                            VaultMetadataLoadResult.Missing,
                            is VaultMetadataLoadResult.Incomplete,
                            -> return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                        }
                    val dek = try {
                        VaultCrypto.unlock(passphrase, metadata)
                    } catch (error: GeneralSecurityException) {
                        return@withLock VaultOutcome.Failure(VaultError.INCORRECT_PASSPHRASE)
                    } catch (error: IllegalArgumentException) {
                        return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }
                    try {
                        synchronized(stateLock) { lastMetadata = metadata }
                        if (openAndInstall(dek, startEpoch)) {
                            VaultOutcome.Success
                        } else {
                            VaultOutcome.Failure(VaultError.LOCKED)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        VaultOutcome.Failure(VaultError.STORAGE)
                    } finally {
                        dek.fill(0)
                    }
                }
            } finally {
                passphrase.fill('\u0000')
            }
        }

    /**
     * Re-wraps the existing DEK under a new passphrase. The database itself is
     * never re-encrypted; only the small wrapped-key envelope changes.
     */
    suspend fun changePassphrase(
        currentPassphrase: CharArray,
        newPassphrase: CharArray,
    ): VaultOutcome = withContext(Dispatchers.Default) {
        try {
            transitionMutex.withLock {
                synchronized(stateLock) {
                    if (_state.value != LockState.Unlocked) {
                        return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }
                }
                if (newPassphrase.size < VaultCrypto.MIN_PASSPHRASE_LENGTH) {
                    return@withLock VaultOutcome.Failure(VaultError.WEAK_PASSPHRASE)
                }
                val metadata = synchronized(stateLock) { lastMetadata }
                    ?: when (val loaded = metadataStore.loadVaultMetadataState()) {
                        is VaultMetadataLoadResult.Valid -> loaded.metadata
                        is VaultMetadataLoadResult.Unreadable -> {
                            return@withLock VaultOutcome.Failure(VaultError.STORAGE)
                        }
                        VaultMetadataLoadResult.Missing,
                        is VaultMetadataLoadResult.Incomplete,
                        -> return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }
                val dek = try {
                    VaultCrypto.unlock(currentPassphrase, metadata)
                } catch (error: GeneralSecurityException) {
                    return@withLock VaultOutcome.Failure(VaultError.INCORRECT_PASSPHRASE)
                } catch (error: IllegalArgumentException) {
                    return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                }
                try {
                    val rewrapped = VaultCrypto.rewrap(newPassphrase, dek)
                    metadataStore.saveVaultMetadata(rewrapped)
                    synchronized(stateLock) { lastMetadata = rewrapped }
                    VaultOutcome.Success
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    VaultOutcome.Failure(VaultError.STORAGE)
                } finally {
                    dek.fill(0)
                }
            }
        } finally {
            currentPassphrase.fill('\u0000')
            newPassphrase.fill('\u0000')
        }
    }

    /**
     * Flips the state to [LockState.Locked] synchronously so the UI unmounts,
     * then closes SQLCipher and clears the key off the main thread. No unlock
     * can reopen the database until this teardown completes.
     */
    fun lock() {
        val signal = CompletableDeferred<Unit>()
        synchronized(stateLock) {
            if (_state.value != LockState.Unlocked) return
            _state.value = if (lastMetadata != null) LockState.Locked else LockState.NoVault
            epoch++
            cancelScheduledWorkLocked()
            backgroundedAt = null
            externalFlowDepth = 0
            teardown = signal
        }
        scope.launch(Dispatchers.IO) {
            runCatching { databaseProvider.close() }
            keyStore.clear()
            synchronized(stateLock) {
                if (teardown === signal) teardown = null
            }
            signal.complete(Unit)
        }
    }

    /**
     * Keeps the vault unlocked while the user is in a system-owned surface
     * (SAF picker, biometric prompt). A hard timeout prevents an indefinite
     * unlock if the flow never returns.
     */
    fun beginExternalFlow() {
        synchronized(stateLock) {
            if (_state.value != LockState.Unlocked) return
            externalFlowDepth++
            autoLockJob?.cancel()
            autoLockJob = null
            externalFlowTimeoutJob?.cancel()
            externalFlowTimeoutJob = scope.launch {
                delay(EXTERNAL_FLOW_TIMEOUT_MS)
                val shouldLock = synchronized(stateLock) {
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
    }

    fun endExternalFlow() {
        synchronized(stateLock) {
            externalFlowDepth = (externalFlowDepth - 1).coerceAtLeast(0)
            if (externalFlowDepth == 0) {
                externalFlowTimeoutJob?.cancel()
                externalFlowTimeoutJob = null
                backgroundedAt = null
                autoLockJob?.cancel()
                autoLockJob = null
            }
        }
    }

    fun onAppBackgrounded() {
        var lockImmediately = false
        synchronized(stateLock) {
            if (_state.value != LockState.Unlocked) return
            if (externalFlowDepth > 0) return
            backgroundedAt = SystemClock.elapsedRealtime()
            val interval = currentSettings.autoLock
            if (interval == AutoLockInterval.IMMEDIATELY) {
                lockImmediately = true
            } else {
                autoLockJob?.cancel()
                autoLockJob = scope.launch {
                    delay(interval.millis)
                    val shouldLock = synchronized(stateLock) {
                        _state.value == LockState.Unlocked &&
                            externalFlowDepth == 0 &&
                            AutoLockPolicy.shouldLock(
                                interval,
                                backgroundedAt,
                                SystemClock.elapsedRealtime(),
                            )
                    }
                    if (shouldLock) lock()
                }
            }
        }
        if (lockImmediately) lock()
    }

    fun onAppForegrounded() {
        var shouldLock = false
        synchronized(stateLock) {
            if (_state.value != LockState.Unlocked) return
            if (externalFlowDepth > 0) return
            autoLockJob?.cancel()
            autoLockJob = null
            val since = backgroundedAt
            backgroundedAt = null
            shouldLock = AutoLockPolicy.shouldLock(
                currentSettings.autoLock,
                since,
                SystemClock.elapsedRealtime(),
            )
        }
        if (shouldLock) lock()
    }

    fun onScreenOff() {
        val unlocked = synchronized(stateLock) { _state.value == LockState.Unlocked }
        if (unlocked) lock()
    }

    fun biometricSupported(): Boolean = biometricVaultKey.isSupported()

    fun biometricEnrolled(): Boolean {
        val metadata = synchronized(stateLock) { biometricMetadata } ?: return false
        return biometricVaultKey.hasKey(metadata.alias)
    }

    /**
     * Stages a fresh auth-per-use Keystore key under the inactive alias and
     * returns the encrypt cipher for BiometricPrompt. The currently enrolled
     * key is untouched until [enableBiometric] succeeds.
     */
    fun prepareBiometricEnrollmentCipher(): Cipher? {
        val activeAlias = synchronized(stateLock) {
            if (_state.value != LockState.Unlocked) return null
            biometricMetadata?.alias
        }
        return try {
            val enrollment = biometricVaultKey.prepareEnrollmentCipher(activeAlias)
            synchronized(stateLock) { pendingBiometricAlias = enrollment.alias }
            enrollment.cipher
        } catch (error: GeneralSecurityException) {
            clearPendingEnrollment()
            null
        } catch (error: RuntimeException) {
            clearPendingEnrollment()
            null
        }
    }

    fun prepareBiometricUnlockCipher(): Cipher? {
        val metadata = synchronized(stateLock) { biometricMetadata } ?: return null
        return try {
            biometricVaultKey.prepareDecryptCipher(metadata.alias, metadata.iv)
        } catch (error: KeyPermanentlyInvalidatedException) {
            null
        } catch (error: GeneralSecurityException) {
            null
        } catch (error: IllegalStateException) {
            null
        }
    }

    suspend fun enableBiometric(cipher: Cipher): Boolean = withContext(Dispatchers.Default) {
        if (!synchronized(stateLock) { _state.value == LockState.Unlocked }) {
            return@withContext false
        }
        val alias = synchronized(stateLock) { pendingBiometricAlias }
            ?: return@withContext false
        val previousAlias = synchronized(stateLock) { biometricMetadata?.alias }
        try {
            val wrapped = keyStore.withKey { dek ->
                biometricVaultKey.wrapDek(cipher, dek, alias)
            }
            metadataStore.saveBiometricMetadata(wrapped)
            synchronized(stateLock) {
                biometricMetadata = wrapped
                pendingBiometricAlias = null
            }
            // The new key is live; only now discard the previous one.
            if (previousAlias != null && previousAlias != alias) {
                runCatching { biometricVaultKey.deleteKey(previousAlias) }
            }
            settingsRepository.setBiometricEnabled(true)
            true
        } catch (error: Throwable) {
            runCatching { biometricVaultKey.deleteKey(alias) }
            synchronized(stateLock) { pendingBiometricAlias = null }
            false
        }
    }

    /** Drops only the staged enrollment key; an active enrollment survives. */
    fun cancelBiometricEnrollment() {
        val alias = synchronized(stateLock) {
            pendingBiometricAlias.also { pendingBiometricAlias = null }
        }
        if (alias != null) {
            runCatching { biometricVaultKey.deleteKey(alias) }
        }
    }

    suspend fun unlockWithBiometric(cipher: Cipher): VaultOutcome =
        withContext(Dispatchers.Default) {
            transitionMutex.withLock {
                val startEpoch = synchronized(stateLock) {
                    if (_state.value == LockState.Unlocked) {
                        return@withLock VaultOutcome.Success
                    }
                    epoch
                }
                val metadata = synchronized(stateLock) { biometricMetadata }
                    ?: return@withLock VaultOutcome.Failure(VaultError.BIOMETRIC_UNAVAILABLE)
                val dek = try {
                    biometricVaultKey.unwrapDek(cipher, metadata)
                } catch (error: Throwable) {
                    return@withLock VaultOutcome.Failure(VaultError.BIOMETRIC_FAILED)
                }
                try {
                    if (openAndInstall(dek, startEpoch)) {
                        VaultOutcome.Success
                    } else {
                        VaultOutcome.Failure(VaultError.STORAGE)
                    }
                } catch (error: Throwable) {
                    VaultOutcome.Failure(VaultError.STORAGE)
                } finally {
                    dek.fill(0)
                }
            }
        }

    suspend fun disableBiometric() = withContext(Dispatchers.IO) {
        runCatching { biometricVaultKey.deleteAllKeys() }
        runCatching { metadataStore.clearBiometricMetadata() }
        synchronized(stateLock) {
            biometricMetadata = null
            pendingBiometricAlias = null
        }
        runCatching { settingsRepository.setBiometricEnabled(false) }
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        transitionMutex.withLock {
            val pendingTeardown = synchronized(stateLock) {
                epoch++
                cancelScheduledWorkLocked()
                externalFlowDepth = 0
                backgroundedAt = null
                _state.value = LockState.Locked
                teardown
            }
            pendingTeardown?.await()
            runCatching { databaseProvider.close() }
            keyStore.clear()
            val metadataCleared = runCatching { metadataStore.clearAll() }.isSuccess
            runCatching { biometricVaultKey.deleteAllKeys() }
            databaseProvider.deleteDatabaseFiles()
            databaseProvider.deleteCache()
            synchronized(stateLock) {
                lastMetadata = null
                biometricMetadata = null
                pendingBiometricAlias = null
                _state.value = if (metadataCleared) LockState.NoVault else LockState.Locked
            }
            metadataCleared
        }
    }

    /**
     * Opens the database, installs the DEK, and publishes [LockState.Unlocked]
     * in one state-locked step. Returns false if a lock() raced this unlock;
     * the database is closed again in that case.
     */
    private suspend fun openAndInstall(dek: ByteArray, startEpoch: Long): Boolean {
        awaitTeardown()
        withContext(Dispatchers.IO) { databaseProvider.open(dek) }
        val accepted = synchronized(stateLock) {
            if (epoch != startEpoch) {
                false
            } else {
                keyStore.install(dek)
                backgroundedAt = null
                autoLockJob?.cancel()
                autoLockJob = null
                _state.value = LockState.Unlocked
                true
            }
        }
        if (!accepted) {
            withContext(Dispatchers.IO) { databaseProvider.close() }
        }
        return accepted
    }

    private suspend fun awaitTeardown() {
        while (true) {
            val pending = synchronized(stateLock) { teardown } ?: return
            pending.await()
        }
    }

    private fun cancelScheduledWorkLocked() {
        autoLockJob?.cancel()
        autoLockJob = null
        externalFlowTimeoutJob?.cancel()
        externalFlowTimeoutJob = null
    }

    private fun clearPendingEnrollment() {
        synchronized(stateLock) { pendingBiometricAlias = null }
    }

    /** Test-only hook so callers can await the asynchronous lock teardown. */
    internal suspend fun awaitTeardownForTest() = awaitTeardown()

    private companion object {
        const val EXTERNAL_FLOW_TIMEOUT_MS = 120_000L
    }
}
