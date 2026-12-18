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
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.coroutines.withTimeoutOrNull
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
class VaultSession internal constructor(
    private val metadataStore: VaultMetadataStore,
    private val settingsRepository: SettingsRepository,
    private val databaseProvider: VaultDatabaseProvider,
    private val keyStore: VaultKeyStore,
    private val biometricVaultKey: BiometricVaultKey,
    private val wipeMarkerStore: WipeMarkerStore,
    private val elapsedRealtime: () -> Long,
    private val externalFlowTimeoutMs: Long = EXTERNAL_FLOW_TIMEOUT_MS,
    private val pendingFlushTimeoutMs: Long = PENDING_FLUSH_TIMEOUT_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : VaultSaveCoordinator {

    @Inject
    constructor(
        metadataStore: VaultMetadataStore,
        settingsRepository: SettingsRepository,
        databaseProvider: VaultDatabaseProvider,
        keyStore: VaultKeyStore,
        biometricVaultKey: BiometricVaultKey,
        wipeMarkerStore: WipeMarkerStore,
    ) : this(
        metadataStore = metadataStore,
        settingsRepository = settingsRepository,
        databaseProvider = databaseProvider,
        keyStore = keyStore,
        biometricVaultKey = biometricVaultKey,
        wipeMarkerStore = wipeMarkerStore,
        elapsedRealtime = { SystemClock.elapsedRealtime() },
        externalFlowTimeoutMs = EXTERNAL_FLOW_TIMEOUT_MS,
        pendingFlushTimeoutMs = PENDING_FLUSH_TIMEOUT_MS,
        ioDispatcher = Dispatchers.IO,
        timerDispatcher = Dispatchers.Default,
        defaultDispatcher = Dispatchers.Default,
    )

    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val timerScope = CoroutineScope(SupervisorJob() + timerDispatcher)

    private val _state = MutableStateFlow<LockState>(LockState.Initializing)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _interruptedSaveNotice = MutableStateFlow(false)
    override val interruptedSaveNotice: StateFlow<Boolean> = _interruptedSaveNotice.asStateFlow()

    private val stateLock = Any()
    private val transitionMutex = Mutex()

    @Volatile
    private var currentSettings = AppSettings()

    private var autoLockJob: Job? = null
    private var backgroundedAt: Long? = null
    private var isForeground: Boolean = true
    private var openingAttemptActive: Boolean = false
    private var lastMetadata: VaultMetadata? = null
    private var biometricMetadata: BiometricMetadata? = null
    private var pendingBiometricAlias: String? = null
    private var biometricUnlockEpoch: Long? = null

    private var externalFlowDepth = 0
    private var externalFlowTimeoutJob: Job? = null

    /** Non-null while the database is closing and the key store is clearing. */
    private var teardown: CompletableDeferred<Unit>? = null

    /** Incremented on every lock/wipe/invalidate so an in-flight unlock can abort. */
    private var epoch = 0L

    /** Incremented each time a new [LockState.Unlocked] session is published. */
    private var unlockEpoch = 0L

    /** Temporarily equals the closing session's [unlockEpoch] while bounded teardown flushes run. */
    private var closingUnlockEpoch: Long? = null

    private var nextFlushRegistrationId = 0L
    private val pendingFlushes = mutableMapOf<Long, MutableMap<Long, suspend () -> Boolean>>()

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
        val wipePending = try {
            withContext(ioDispatcher) { wipeMarkerStore.isWipePending() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            synchronized(stateLock) {
                lastMetadata = null
                biometricMetadata = null
                _state.value = LockState.StorageError(VaultStorageError.UNREADABLE_STORAGE)
            }
            return
        }
        if (wipePending) {
            executeWipeLocked()
            return
        }

        try {
            currentSettings = settingsRepository.current()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Keep default settings if preferences read fails.
        }
        val metadataState = metadataStore.loadVaultMetadataState()
        val hasDb = try {
            withContext(ioDispatcher) { databaseProvider.hasDatabaseFiles() }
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
        withContext(defaultDispatcher) {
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
                        withContext(ioDispatcher) { databaseProvider.hasDatabaseFiles() }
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
                                withContext(NonCancellable + ioDispatcher) {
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
        withContext(defaultDispatcher) {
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
    ): VaultOutcome = withContext(defaultDispatcher) {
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

    override fun currentUnlockEpoch(): Long? = synchronized(stateLock) {
        if (_state.value == LockState.Unlocked) unlockEpoch else null
    }

    override fun isSessionEpochActive(expectedUnlockEpoch: Long): Boolean = synchronized(stateLock) {
        (_state.value == LockState.Unlocked && unlockEpoch == expectedUnlockEpoch) ||
            closingUnlockEpoch == expectedUnlockEpoch
    }

    override fun registerPendingFlush(
        expectedUnlockEpoch: Long,
        flush: suspend () -> Boolean,
    ): () -> Unit {
        val registrationId = synchronized(stateLock) {
            if (_state.value != LockState.Unlocked || unlockEpoch != expectedUnlockEpoch) {
                return {}
            }
            val id = ++nextFlushRegistrationId
            pendingFlushes.getOrPut(expectedUnlockEpoch) { linkedMapOf() }[id] = flush
            id
        }
        return {
            synchronized(stateLock) {
                val map = pendingFlushes[expectedUnlockEpoch]
                map?.remove(registrationId)
                if (map?.isEmpty() == true) {
                    pendingFlushes.remove(expectedUnlockEpoch)
                }
            }
        }
    }

    override fun recordInterruptedSave() {
        _interruptedSaveNotice.value = true
    }

    override fun acknowledgeInterruptedSave() {
        _interruptedSaveNotice.value = false
    }

    /**
     * Flips the state to [LockState.Locked] synchronously so the UI unmounts,
     * runs any bounded pending editor flush, then closes SQLCipher and clears
     * the key off the main thread. Also invalidates any pending unlock, create,
     * or biometric prompt attempt.
     */
    fun lock() {
        var signal: CompletableDeferred<Unit>? = null
        var flushes: List<suspend () -> Boolean> = emptyList()
        var closingEpoch: Long? = null
        synchronized(stateLock) {
            epoch++
            biometricUnlockEpoch = null
            cancelScheduledWorkLocked()
            backgroundedAt = null
            externalFlowDepth = 0
            if (_state.value != LockState.Unlocked) return
            closingEpoch = unlockEpoch
            closingUnlockEpoch = closingEpoch
            flushes = pendingFlushes.remove(closingEpoch)?.values?.toList().orEmpty()
            _state.value = if (lastMetadata != null) LockState.Locked else LockState.NoVault
            signal = CompletableDeferred<Unit>().also { teardown = it }
        }
        val closeSignal = signal ?: return
        ioScope.launch {
            try {
                if (flushes.isNotEmpty()) {
                    val flushedAll = withTimeoutOrNull(pendingFlushTimeoutMs) {
                        var allSucceeded = true
                        for (flush in flushes) {
                            val ok = try {
                                flush()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                false
                            }
                            if (!ok) allSucceeded = false
                        }
                        allSucceeded
                    } ?: false
                    if (!flushedAll) {
                        _interruptedSaveNotice.value = true
                    }
                }
            } finally {
                synchronized(stateLock) {
                    if (closingUnlockEpoch == closingEpoch) {
                        closingUnlockEpoch = null
                    }
                }
                runCatching { databaseProvider.close() }
                keyStore.clear()
                synchronized(stateLock) {
                    if (teardown === closeSignal) teardown = null
                }
                closeSignal.complete(Unit)
            }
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
            externalFlowTimeoutJob = timerScope.launch {
                delay(externalFlowTimeoutMs)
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
        var lockNow = false
        synchronized(stateLock) {
            isForeground = false
            if (externalFlowDepth > 0) return
            backgroundedAt = elapsedRealtime()
            val interval = currentSettings.autoLock
            if (interval == AutoLockInterval.IMMEDIATELY) {
                if (_state.value == LockState.Unlocked) {
                    lockNow = true
                } else {
                    epoch++
                    biometricUnlockEpoch = null
                }
            } else if (_state.value == LockState.Unlocked || openingAttemptActive) {
                scheduleAutoLockLocked(interval, interval.millis)
            }
        }
        if (lockNow) lock()
    }

    fun onAppForegrounded() {
        var shouldLock = false
        synchronized(stateLock) {
            isForeground = true
            if (externalFlowDepth > 0) return
            autoLockJob?.cancel()
            autoLockJob = null
            val since = backgroundedAt
            backgroundedAt = null
            shouldLock = AutoLockPolicy.shouldLock(
                currentSettings.autoLock,
                since,
                elapsedRealtime(),
            )
        }
        if (shouldLock) lock()
    }

    fun onScreenOff() {
        lock()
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
        val (metadata, capturedEpoch) = synchronized(stateLock) {
            if (_state.value != LockState.Locked) return null
            val meta = biometricMetadata ?: return null
            meta to epoch
        }
        return try {
            val cipher = biometricVaultKey.prepareDecryptCipher(metadata.alias, metadata.iv)
            synchronized(stateLock) {
                if (_state.value == LockState.Locked && epoch == capturedEpoch) {
                    biometricUnlockEpoch = capturedEpoch
                    cipher
                } else {
                    null
                }
            }
        } catch (error: KeyPermanentlyInvalidatedException) {
            null
        } catch (error: GeneralSecurityException) {
            null
        } catch (error: IllegalStateException) {
            null
        }
    }

    suspend fun enableBiometric(cipher: Cipher): Boolean = withContext(defaultDispatcher) {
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
        withContext(defaultDispatcher) {
            transitionMutex.withLock {
                val startEpoch = synchronized(stateLock) {
                    if (_state.value == LockState.Unlocked) {
                        return@withLock VaultOutcome.Success
                    }
                    if (_state.value != LockState.Locked) {
                        return@withLock VaultOutcome.Failure(VaultError.INVALID_VAULT)
                    }
                    val captured = biometricUnlockEpoch
                    biometricUnlockEpoch = null
                    if (captured == null ||
                        captured != epoch ||
                        !isAttemptStillValidLocked(epoch)
                    ) {
                        return@withLock VaultOutcome.Failure(VaultError.LOCKED)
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
        }

    suspend fun disableBiometric() = withContext(ioDispatcher) {
        runCatching { biometricVaultKey.deleteAllKeys() }
        runCatching { metadataStore.clearBiometricMetadata() }
        synchronized(stateLock) {
            biometricMetadata = null
            pendingBiometricAlias = null
        }
        runCatching { settingsRepository.setBiometricEnabled(false) }
    }

    /**
     * Launches a confirmed wipe on the session's own scope so it runs to
     * completion even after the Settings UI unmounts.
     */
    fun startWipe() {
        ioScope.launch { wipeAllData() }
    }

    suspend fun wipeAllData(): Boolean = withContext(NonCancellable + ioDispatcher) {
        transitionMutex.withLock {
            executeWipeLocked()
        }
    }

    private suspend fun executeWipeLocked(): Boolean = withContext(NonCancellable + ioDispatcher) {
        val pendingTeardown = synchronized(stateLock) {
            epoch++
            biometricUnlockEpoch = null
            cancelScheduledWorkLocked()
            externalFlowDepth = 0
            backgroundedAt = null
            pendingFlushes.clear()
            closingUnlockEpoch = null
            _interruptedSaveNotice.value = false
            _state.value = LockState.Wiping
            teardown
        }
        pendingTeardown?.await()

        val markerReady = try {
            if (!wipeMarkerStore.isWipePending()) {
                wipeMarkerStore.markWipeStarted()
            }
            wipeMarkerStore.isWipePending()
        } catch (_: Throwable) {
            false
        }
        if (!markerReady) {
            synchronized(stateLock) {
                _state.value = LockState.WipeIncomplete(setOf(WipeTarget.MARKER))
            }
            return@withContext false
        }

        val dbClosed = runCatching { databaseProvider.close() }.isSuccess &&
            !databaseProvider.isOpen()
        keyStore.clear()

        val failed = mutableSetOf<WipeTarget>()
        val prefsCleared = runCatching { metadataStore.clearAll() }.isSuccess
        if (!prefsCleared) failed += WipeTarget.PREFERENCES

        val biometricCleared = runCatching { biometricVaultKey.deleteAllKeys() }.getOrDefault(false)
        if (!biometricCleared) failed += WipeTarget.BIOMETRIC_KEYS

        val dbDeleted = dbClosed &&
            runCatching { databaseProvider.deleteDatabaseFiles() }.getOrDefault(false)
        if (!dbDeleted) failed += WipeTarget.DATABASE

        val cacheDeleted = runCatching { databaseProvider.deleteCache() }.getOrDefault(false)
        if (!cacheDeleted) failed += WipeTarget.CACHE

        if (failed.isEmpty()) {
            val markerCleared = runCatching { wipeMarkerStore.clearWipeMarker() }.getOrDefault(false)
            if (!markerCleared) failed += WipeTarget.MARKER
        }

        synchronized(stateLock) {
            if (WipeTarget.PREFERENCES !in failed) {
                lastMetadata = null
            }
            if (WipeTarget.PREFERENCES !in failed && WipeTarget.BIOMETRIC_KEYS !in failed) {
                biometricMetadata = null
            }
            pendingBiometricAlias = null
            _state.value = if (failed.isEmpty()) {
                LockState.NoVault
            } else {
                LockState.WipeIncomplete(failed.toSet())
            }
        }
        failed.isEmpty()
    }

    /**
     * Opens the database, installs the DEK, and publishes [LockState.Unlocked]
     * in one state-locked step. Returns false if a lock event or expired
     * background window invalidated [startEpoch]; the database is closed again.
     */
    private suspend fun openAndInstall(dek: ByteArray, startEpoch: Long): Boolean {
        synchronized(stateLock) { openingAttemptActive = true }
        var openedInAttempt = false
        try {
            awaitTeardown()
            val validBeforeOpen = synchronized(stateLock) { isAttemptStillValidLocked(startEpoch) }
            if (!validBeforeOpen) return false

            withContext(ioDispatcher) {
                databaseProvider.open(dek)
                openedInAttempt = true
            }

            val accepted = synchronized(stateLock) {
                if (!isAttemptStillValidLocked(startEpoch)) {
                    false
                } else {
                    keyStore.install(dek)
                    unlockEpoch++
                    val since = backgroundedAt
                    if (!isForeground && since != null && externalFlowDepth == 0) {
                        val interval = currentSettings.autoLock
                        val remaining = (interval.millis - (elapsedRealtime() - since))
                            .coerceAtLeast(0L)
                        scheduleAutoLockLocked(interval, remaining)
                    } else {
                        backgroundedAt = null
                        autoLockJob?.cancel()
                        autoLockJob = null
                    }
                    _state.value = LockState.Unlocked
                    true
                }
            }
            if (!accepted) {
                withContext(NonCancellable + ioDispatcher) {
                    runCatching { databaseProvider.close() }
                }
            }
            return accepted
        } catch (cancelled: CancellationException) {
            if (synchronized(stateLock) { _state.value != LockState.Unlocked }) {
                withContext(NonCancellable + ioDispatcher) {
                    if (openedInAttempt || databaseProvider.isOpen()) {
                        runCatching { databaseProvider.close() }
                    }
                }
            }
            throw cancelled
        } finally {
            synchronized(stateLock) { openingAttemptActive = false }
        }
    }

    private fun isAttemptStillValidLocked(startEpoch: Long): Boolean {
        if (epoch != startEpoch) return false
        if (!isForeground && externalFlowDepth == 0) {
            val interval = currentSettings.autoLock
            if (interval == AutoLockInterval.IMMEDIATELY ||
                AutoLockPolicy.shouldLock(interval, backgroundedAt, elapsedRealtime())
            ) {
                return false
            }
        }
        return true
    }

    private fun scheduleAutoLockLocked(interval: AutoLockInterval, delayMs: Long) {
        autoLockJob?.cancel()
        autoLockJob = timerScope.launch {
            delay(delayMs.coerceAtLeast(0L))
            val shouldLock = synchronized(stateLock) {
                (_state.value == LockState.Unlocked || openingAttemptActive) &&
                    !isForeground &&
                    externalFlowDepth == 0 &&
                    AutoLockPolicy.shouldLock(
                        interval,
                        backgroundedAt,
                        elapsedRealtime(),
                    )
            }
            if (shouldLock) lock()
        }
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
        const val PENDING_FLUSH_TIMEOUT_MS = 1_500L
    }
}
