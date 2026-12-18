package com.cairn.notes.core.session

import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.EnrollmentCipher
import com.cairn.notes.core.crypto.VaultCrypto
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.data.local.VaultDatabaseProvider
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.model.VaultMetadataLoadResult
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class VaultSessionTest {

    private val passphrase = "correct horse battery staple".toCharArray()

    @Test
    fun `lock closes the database and unlock reopens it`() = runTest {
        val db = FakeDatabaseProvider()
        val keyStore = VaultKeyStore()
        val session = newSession(db = db, keyStore = keyStore)
        session.initialize()
        assertEquals(LockState.NoVault, session.state.value)

        assertTrue(session.createVault(passphrase.copyOf()) is VaultOutcome.Success)
        assertEquals(LockState.Unlocked, session.state.value)
        assertTrue(db.isOpen())
        assertTrue(keyStore.isUnlocked())

        session.lock()
        assertEquals(LockState.Locked, session.state.value)
        session.awaitTeardownForTest()
        assertFalse(db.isOpen())
        assertFalse(keyStore.isUnlocked())

        val wrong = session.unlock("wrong passphrase".toCharArray())
        assertTrue(
            wrong is VaultOutcome.Failure && wrong.error == VaultError.INCORRECT_PASSPHRASE,
        )
        assertEquals(LockState.Locked, session.state.value)

        assertTrue(session.unlock(passphrase.copyOf()) is VaultOutcome.Success)
        assertEquals(LockState.Unlocked, session.state.value)
        assertTrue(db.isOpen())
    }

    @Test
    fun `screen off locks without touching the caller thread`() = runTest {
        val db = FakeDatabaseProvider()
        val session = newSession(db = db)
        session.initialize()
        session.createVault(passphrase.copyOf())

        session.onScreenOff()
        assertEquals(LockState.Locked, session.state.value)
        session.awaitTeardownForTest()
        assertFalse(db.isOpen())
    }

    @Test
    fun `external flow suppresses background auto-lock until it ends`() = runTest {
        val db = FakeDatabaseProvider()
        val session = newSession(db = db)
        session.initialize()
        session.createVault(passphrase.copyOf())

        session.beginExternalFlow()
        session.onAppBackgrounded()
        assertEquals(LockState.Unlocked, session.state.value)

        session.endExternalFlow()
        session.onAppBackgrounded()
        assertEquals(LockState.Locked, session.state.value)
        session.awaitTeardownForTest()
        assertFalse(db.isOpen())
    }

    @Test
    fun `changePassphrase rewraps the DEK and zeroes both inputs`() = runTest {
        val metadataStore = FakeMetadataStore()
        val session = newSession(metadataStore = metadataStore)
        session.initialize()
        session.createVault(passphrase.copyOf())
        val before = metadataStore.vault ?: error("metadata missing")

        val current = passphrase.copyOf()
        val newPassphrase = "a different long passphrase".toCharArray()
        val outcome = session.changePassphrase(current, newPassphrase)
        assertTrue(outcome is VaultOutcome.Success)
        assertTrue(current.all { it == '\u0000' })
        assertTrue(newPassphrase.all { it == '\u0000' })

        val after = metadataStore.vault ?: error("metadata missing")
        assertEquals(VaultCrypto.VERSION, after.version)
        assertFalse(before.wrappedDek.contentEquals(after.wrappedDek))

        session.lock()
        session.awaitTeardownForTest()

        val oldOutcome = session.unlock(passphrase.copyOf())
        assertTrue(
            oldOutcome is VaultOutcome.Failure &&
                oldOutcome.error == VaultError.INCORRECT_PASSPHRASE,
        )
        assertTrue(
            session.unlock("a different long passphrase".toCharArray()) is VaultOutcome.Success,
        )
    }

    @Test
    fun `changePassphrase rejects an incorrect current passphrase`() = runTest {
        val metadataStore = FakeMetadataStore()
        val session = newSession(metadataStore = metadataStore)
        session.initialize()
        session.createVault(passphrase.copyOf())
        val before = metadataStore.vault ?: error("metadata missing")

        val current = "wrong current passphrase".toCharArray()
        val newPassphrase = "a different long passphrase".toCharArray()
        val outcome = session.changePassphrase(current, newPassphrase)
        assertTrue(
            outcome is VaultOutcome.Failure &&
                outcome.error == VaultError.INCORRECT_PASSPHRASE,
        )
        assertTrue(current.all { it == '\u0000' })
        assertTrue(newPassphrase.all { it == '\u0000' })
        val after = metadataStore.vault ?: error("metadata missing")
        assertArrayEquals(before.wrappedDek, after.wrappedDek)
        assertEquals(LockState.Unlocked, session.state.value)
    }

    @Test
    fun `changePassphrase rejects a short new passphrase`() = runTest {
        val metadataStore = FakeMetadataStore()
        val session = newSession(metadataStore = metadataStore)
        session.initialize()
        session.createVault(passphrase.copyOf())
        val before = metadataStore.vault ?: error("metadata missing")

        val current = passphrase.copyOf()
        val short = "short".toCharArray()
        val outcome = session.changePassphrase(current, short)
        assertTrue(
            outcome is VaultOutcome.Failure && outcome.error == VaultError.WEAK_PASSPHRASE,
        )
        assertTrue(current.all { it == '\u0000' })
        assertTrue(short.all { it == '\u0000' })
        val after = metadataStore.vault ?: error("metadata missing")
        assertArrayEquals(before.wrappedDek, after.wrappedDek)
    }

    @Test
    fun `cancelling staged biometric enrollment preserves the active key`() = runTest {
        val biometric = FakeBiometricVaultKey()
        val session = newSession(biometric = biometric)
        session.initialize()
        session.createVault(passphrase.copyOf())

        val firstCipher = requireNotNull(session.prepareBiometricEnrollmentCipher())
        assertTrue(session.enableBiometric(firstCipher))
        assertEquals(FakeBiometricVaultKey.ALIAS_V1, biometric.activeAlias)
        assertTrue(session.biometricEnrolled())

        requireNotNull(session.prepareBiometricEnrollmentCipher())
        assertEquals(FakeBiometricVaultKey.ALIAS_V2, biometric.stagedAlias)
        session.cancelBiometricEnrollment()

        assertTrue(session.biometricEnrolled())
        assertEquals(FakeBiometricVaultKey.ALIAS_V1, biometric.activeAlias)
        assertTrue(biometric.hasKey(FakeBiometricVaultKey.ALIAS_V1))
        assertFalse(biometric.hasKey(FakeBiometricVaultKey.ALIAS_V2))
    }

    @Test
    fun `unreadable metadata preserves original wrapper and recovers on retry`() = runTest {
        val original = VaultCrypto.create(passphrase.copyOf())
        original.dek.fill(0)
        val originalSalt = original.metadata.salt.copyOf()
        val originalWrapped = original.metadata.wrappedDek.copyOf()

        val metadataStore = FakeMetadataStore().apply {
            vault = original.metadata
            nextLoadResult = VaultMetadataLoadResult.Unreadable(IOException("transient error"))
        }
        val db = FakeDatabaseProvider().apply { filesPresent = true }
        val session = newSession(metadataStore = metadataStore, db = db)

        session.initialize()
        assertEquals(
            LockState.StorageError(VaultStorageError.UNREADABLE_STORAGE),
            session.state.value,
        )
        // Attempting createVault while in StorageError must fail without overwriting metadata.
        val createAttempt = session.createVault("new passphrase 123".toCharArray())
        assertTrue(createAttempt is VaultOutcome.Failure && createAttempt.error == VaultError.INVALID_VAULT)
        assertArrayEquals(originalSalt, metadataStore.vault!!.salt)
        assertArrayEquals(originalWrapped, metadataStore.vault!!.wrappedDek)

        // Retry succeeds once storage recovers, and original passphrase unlocks.
        session.retryInitialize()
        assertEquals(LockState.Locked, session.state.value)
        assertTrue(session.unlock(passphrase.copyOf()) is VaultOutcome.Success)
        assertEquals(LockState.Unlocked, session.state.value)
    }

    @Test
    fun `incomplete metadata and orphaned database refuse first-run setup`() = runTest {
        val metadataStore = FakeMetadataStore().apply {
            nextLoadResult = VaultMetadataLoadResult.Incomplete("missing wrapped key")
        }
        val session = newSession(metadataStore = metadataStore)
        session.initialize()
        assertEquals(
            LockState.StorageError(VaultStorageError.CORRUPTED_METADATA),
            session.state.value,
        )

        val dbOnlyStore = FakeMetadataStore()
        val dbOnlyProvider = FakeDatabaseProvider().apply { filesPresent = true }
        val dbOnlySession = newSession(metadataStore = dbOnlyStore, db = dbOnlyProvider)
        dbOnlySession.initialize()
        assertEquals(
            LockState.StorageError(VaultStorageError.DATABASE_WITHOUT_METADATA),
            dbOnlySession.state.value,
        )
    }

    @Test
    fun `double createVault submission does not overwrite existing metadata`() = runTest {
        val metadataStore = FakeMetadataStore()
        val db = FakeDatabaseProvider()
        val session = newSession(metadataStore = metadataStore, db = db)
        session.initialize()

        assertTrue(session.createVault(passphrase.copyOf()) is VaultOutcome.Success)
        val firstMetadata = metadataStore.vault!!.copy(
            salt = metadataStore.vault!!.salt.copyOf(),
            wrappedDek = metadataStore.vault!!.wrappedDek.copyOf(),
        )

        val second = session.createVault("another long passphrase".toCharArray())
        assertTrue(second is VaultOutcome.Failure && second.error == VaultError.INVALID_VAULT)
        assertEquals(firstMetadata, metadataStore.vault)
    }

    @Test
    fun `interrupted first setup leaves recoverable vault or clean rollback`() = runTest {
        // Case A: open fails before DB file exists -> metadata rolled back cleanly to NoVault.
        val storeA = FakeMetadataStore()
        val dbA = FakeDatabaseProvider().apply { failNextOpen = IOException("disk full") }
        val sessionA = newSession(metadataStore = storeA, db = dbA)
        sessionA.initialize()
        val failedCreate = sessionA.createVault(passphrase.copyOf())
        assertTrue(failedCreate is VaultOutcome.Failure && failedCreate.error == VaultError.STORAGE)
        assertEquals(LockState.NoVault, sessionA.state.value)
        assertEquals(null, storeA.vault)

        // Case B: process stopped after metadata persisted (before DB opened) -> next startup shows Locked and unlocks.
        val storeB = FakeMetadataStore()
        val created = VaultCrypto.create(passphrase.copyOf())
        created.dek.fill(0)
        storeB.vault = created.metadata
        val dbB = FakeDatabaseProvider()
        val sessionB = newSession(metadataStore = storeB, db = dbB)
        sessionB.initialize()
        assertEquals(LockState.Locked, sessionB.state.value)
        assertTrue(sessionB.unlock(passphrase.copyOf()) is VaultOutcome.Success)
        assertTrue(dbB.isOpen())
    }

    @Test
    fun `cancellation propagates from initialize`() = runTest {
        val metadataStore = FakeMetadataStore().apply {
            loadException = CancellationException("cancelled")
        }
        val session = newSession(metadataStore = metadataStore)
        var thrown = false
        try {
            session.initialize()
        } catch (_: CancellationException) {
            thrown = true
        }
        assertTrue(thrown)
        assertEquals(LockState.Initializing, session.state.value)
    }

    @Test
    fun `screen off during createVault open prevents unlock and leaves recoverable locked vault`() =
        runTest {
            val db = FakeDatabaseProvider()
            val keyStore = VaultKeyStore()
            val session = newSession(db = db, keyStore = keyStore)
            session.initialize()

            db.pauseNextOpen()
            val createDeferred = async { session.createVault(passphrase.copyOf()) }
            db.awaitOpenEntered()

            session.onScreenOff()
            db.resumeOpen()

            val outcome = createDeferred.await()
            assertEquals(VaultOutcome.Failure(VaultError.LOCKED), outcome)
            assertEquals(LockState.Locked, session.state.value)
            assertFalse(db.isOpen())
            assertFalse(keyStore.isUnlocked())

            assertEquals(VaultOutcome.Success, session.unlock(passphrase.copyOf()))
            assertEquals(LockState.Unlocked, session.state.value)
            assertTrue(db.isOpen())
        }

    @Test
    fun `immediate background lock during password unlock closes database and stays locked`() =
        runTest {
            val db = FakeDatabaseProvider()
            val keyStore = VaultKeyStore()
            val session = newSession(db = db, keyStore = keyStore)
            session.initialize()
            assertEquals(VaultOutcome.Success, session.createVault(passphrase.copyOf()))
            session.lock()
            session.awaitTeardownForTest()

            db.pauseNextOpen()
            val unlockDeferred = async { session.unlock(passphrase.copyOf()) }
            db.awaitOpenEntered()

            session.onAppBackgrounded()
            db.resumeOpen()

            val outcome = unlockDeferred.await()
            assertEquals(VaultOutcome.Failure(VaultError.LOCKED), outcome)
            assertEquals(LockState.Locked, session.state.value)
            assertFalse(db.isOpen())
            assertFalse(keyStore.isUnlocked())

            session.onAppForegrounded()
            assertEquals(VaultOutcome.Success, session.unlock(passphrase.copyOf()))
            assertEquals(LockState.Unlocked, session.state.value)
        }

    @Test
    fun `screen off during biometric prompt or database open blocks biometric unlock`() =
        runTest {
            val db = FakeDatabaseProvider()
            val keyStore = VaultKeyStore()
            val biometric = FakeBiometricVaultKey()
            val session = newSession(db = db, keyStore = keyStore, biometric = biometric)
            session.initialize()
            assertEquals(VaultOutcome.Success, session.createVault(passphrase.copyOf()))
            val enrollCipher = requireNotNull(session.prepareBiometricEnrollmentCipher())
            assertTrue(session.enableBiometric(enrollCipher))
            session.lock()
            session.awaitTeardownForTest()

            // Case A: screen off before biometric prompt callback executes.
            val staleCipher = requireNotNull(session.prepareBiometricUnlockCipher())
            session.onScreenOff()
            val preOpenOutcome = session.unlockWithBiometric(staleCipher)
            assertEquals(VaultOutcome.Failure(VaultError.LOCKED), preOpenOutcome)
            assertEquals(LockState.Locked, session.state.value)
            assertFalse(db.isOpen())

            // Case B: screen off while DB is opening during biometric unlock.
            val liveCipher = requireNotNull(session.prepareBiometricUnlockCipher())
            db.pauseNextOpen()
            val bioDeferred = async { session.unlockWithBiometric(liveCipher) }
            db.awaitOpenEntered()

            session.onScreenOff()
            db.resumeOpen()

            val midOpenOutcome = bioDeferred.await()
            assertEquals(VaultOutcome.Failure(VaultError.LOCKED), midOpenOutcome)
            assertEquals(LockState.Locked, session.state.value)
            assertFalse(db.isOpen())
            assertFalse(keyStore.isUnlocked())

            // Next biometric unlock succeeds cleanly.
            val freshCipher = requireNotNull(session.prepareBiometricUnlockCipher())
            assertEquals(VaultOutcome.Success, session.unlockWithBiometric(freshCipher))
            assertEquals(LockState.Unlocked, session.state.value)
        }

    @Test
    fun `cancelling unlock mid-open closes database and clears keys`() = runTest {
        val db = FakeDatabaseProvider()
        val keyStore = VaultKeyStore()
        val session = newSession(db = db, keyStore = keyStore)
        session.initialize()
        assertTrue(session.createVault(passphrase.copyOf()) is VaultOutcome.Success)
        session.lock()
        session.awaitTeardownForTest()

        db.pauseNextOpen()
        val unlockJob = async { session.unlock(passphrase.copyOf()) }
        db.awaitOpenEntered()

        unlockJob.cancel()
        db.resumeOpen()
        runCatching { unlockJob.await() }

        assertEquals(LockState.Locked, session.state.value)
        assertFalse(db.isOpen())
        assertFalse(keyStore.isUnlocked())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `delayed auto-lock respects elapsed time across background open and timeout`() = runTest {
        var now = 1_000L
        val timerDispatcher = StandardTestDispatcher(testScheduler)
        val settings = FakeSettingsRepository()
        settings.setAutoLock(AutoLockInterval.ONE_MINUTE)
        val db = FakeDatabaseProvider()
        val keyStore = VaultKeyStore()
        val session = newSession(
            settings = settings,
            db = db,
            keyStore = keyStore,
            elapsedRealtime = { now },
            timerDispatcher = timerDispatcher,
        )
        session.initialize()
        assertTrue(session.createVault(passphrase.copyOf()) is VaultOutcome.Success)
        session.lock()
        session.awaitTeardownForTest()

        // Case A: backgrounded during open, open completes before 60s -> stays unlocked until 60s expires.
        db.pauseNextOpen()
        val unlock1 = async { session.unlock(passphrase.copyOf()) }
        db.awaitOpenEntered()
        session.onAppBackgrounded()
        now += 10_000L
        db.resumeOpen()
        assertEquals(VaultOutcome.Success, unlock1.await())
        assertEquals(LockState.Unlocked, session.state.value)

        now += 50_000L
        advanceTimeBy(50_000L)
        runCurrent()
        assertEquals(LockState.Locked, session.state.value)
        session.awaitTeardownForTest()
        assertFalse(db.isOpen())

        // Case B: backgrounded during open, >60s elapses before open finishes -> open rejected.
        session.onAppForegrounded()
        db.pauseNextOpen()
        val unlock2 = async { session.unlock(passphrase.copyOf()) }
        db.awaitOpenEntered()
        session.onAppBackgrounded()
        now += AutoLockInterval.ONE_MINUTE.millis
        db.resumeOpen()
        val outcome2 = unlock2.await()
        assertTrue(outcome2 is VaultOutcome.Failure && outcome2.error == VaultError.LOCKED)
        assertEquals(LockState.Locked, session.state.value)
        assertFalse(db.isOpen())
        assertFalse(keyStore.isUnlocked())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `external flow timeout locks vault automatically`() = runTest {
        val timerDispatcher = StandardTestDispatcher(testScheduler)
        val db = FakeDatabaseProvider()
        val keyStore = VaultKeyStore()
        val session = newSession(
            db = db,
            keyStore = keyStore,
            externalFlowTimeoutMs = 5_000L,
            timerDispatcher = timerDispatcher,
        )
        session.initialize()
        assertTrue(session.createVault(passphrase.copyOf()) is VaultOutcome.Success)

        session.beginExternalFlow()
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(LockState.Unlocked, session.state.value)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(LockState.Locked, session.state.value)
        session.awaitTeardownForTest()
        assertFalse(db.isOpen())
        assertFalse(keyStore.isUnlocked())
    }

    @Test
    fun `wipe verifies every target and retries incomplete cleanup cleanly`() = runTest {
        val metadataStore = FakeMetadataStore()
        val db = FakeDatabaseProvider()
        val keyStore = VaultKeyStore()
        val biometric = FakeBiometricVaultKey()
        val markerStore = FakeWipeMarkerStore()
        val session = newSession(
            metadataStore = metadataStore,
            db = db,
            keyStore = keyStore,
            biometric = biometric,
            wipeMarkerStore = markerStore,
        )
        session.initialize()
        assertEquals(VaultOutcome.Success, session.createVault(passphrase.copyOf()))
        val bioCipher = requireNotNull(session.prepareBiometricEnrollmentCipher())
        assertTrue(session.enableBiometric(bioCipher))

        // Failure in Keystore alias deletion leaves WipeIncomplete and preserves marker.
        biometric.failDeleteAllKeys = true
        assertFalse(session.wipeAllData())
        assertEquals(
            LockState.WipeIncomplete(setOf(WipeTarget.BIOMETRIC_KEYS)),
            session.state.value,
        )
        assertTrue(markerStore.isWipePending())
        assertFalse(db.isOpen())
        assertFalse(keyStore.isUnlocked())
        assertFalse(db.hasDatabaseFiles())

        // Cannot create a new vault while wipe is incomplete.
        val blockedCreate = session.createVault("another long passphrase".toCharArray())
        assertTrue(blockedCreate is VaultOutcome.Failure && blockedCreate.error == VaultError.INVALID_VAULT)

        // Retrying succeeds once Keystore deletion works; already-absent targets stay complete.
        biometric.failDeleteAllKeys = false
        assertTrue(session.wipeAllData())
        assertEquals(LockState.NoVault, session.state.value)
        assertFalse(markerStore.isWipePending())
        assertFalse(biometric.hasKey(FakeBiometricVaultKey.ALIAS_V1))
        assertFalse(biometric.hasKey(FakeBiometricVaultKey.ALIAS_V2))

        // A fresh vault can be created, locked, and reopened after wipe.
        val freshPassphrase = "fresh passphrase 123".toCharArray()
        assertEquals(VaultOutcome.Success, session.createVault(freshPassphrase.copyOf()))
        session.lock()
        session.awaitTeardownForTest()
        assertEquals(VaultOutcome.Success, session.unlock(freshPassphrase))
    }

    @Test
    fun `wipe reports failures in preferences, database, cache, and marker independently`() =
        runTest {
            val metadataStore = FakeMetadataStore().apply { failClearAll = IOException("prefs locked") }
            val db = FakeDatabaseProvider().apply {
                failDeleteDatabase = true
                failDeleteCache = true
            }
            val markerStore = FakeWipeMarkerStore()
            val session = newSession(
                metadataStore = metadataStore,
                db = db,
                wipeMarkerStore = markerStore,
            )
            session.initialize()
            assertEquals(VaultOutcome.Success, session.createVault(passphrase.copyOf()))

            assertFalse(session.wipeAllData())
            assertEquals(
                LockState.WipeIncomplete(
                    setOf(WipeTarget.PREFERENCES, WipeTarget.DATABASE, WipeTarget.CACHE),
                ),
                session.state.value,
            )
            assertTrue(markerStore.isWipePending())

            metadataStore.failClearAll = null
            db.failDeleteDatabase = false
            db.failDeleteCache = false
            markerStore.failClear = true
            assertFalse(session.wipeAllData())
            assertEquals(LockState.WipeIncomplete(setOf(WipeTarget.MARKER)), session.state.value)

            markerStore.failClear = false
            assertTrue(session.wipeAllData())
            assertEquals(LockState.NoVault, session.state.value)
            assertFalse(markerStore.isWipePending())
        }

    @Test
    fun `interrupted wipe resumes automatically on next startup`() = runTest {
        val metadataStore = FakeMetadataStore()
        val db = FakeDatabaseProvider()
        val biometric = FakeBiometricVaultKey()
        val markerStore = FakeWipeMarkerStore()

        val initialSession = newSession(
            metadataStore = metadataStore,
            db = db,
            biometric = biometric,
            wipeMarkerStore = markerStore,
        )
        initialSession.initialize()
        assertEquals(VaultOutcome.Success, initialSession.createVault(passphrase.copyOf()))
        // Simulate process death mid-wipe (marker exists, leftover data still present).
        markerStore.markWipeStarted()

        val restartedSession = newSession(
            metadataStore = metadataStore,
            db = db,
            biometric = biometric,
            wipeMarkerStore = markerStore,
        )
        restartedSession.initialize()

        assertEquals(LockState.NoVault, restartedSession.state.value)
        assertFalse(markerStore.isWipePending())
        assertFalse(db.hasDatabaseFiles())
        assertEquals(null, metadataStore.vault)
    }

    @Test
    fun `screen off flushes pending editor save before closing database and surfaces timeout notice`() =
        runTest {
            val db = FakeDatabaseProvider()
            val keyStore = VaultKeyStore()
            val session = newSession(
                db = db,
                keyStore = keyStore,
                pendingFlushTimeoutMs = 100L,
            )
            session.initialize()
            assertEquals(VaultOutcome.Success, session.createVault(passphrase.copyOf()))

            val epoch1 = requireNotNull(session.currentUnlockEpoch())
            var wroteWhileOpen = false
            session.registerPendingFlush(epoch1) {
                assertTrue(session.isSessionEpochActive(epoch1))
                wroteWhileOpen = db.isOpen()
                true
            }

            session.onScreenOff()
            assertEquals(LockState.Locked, session.state.value)
            session.awaitTeardownForTest()
            assertTrue(wroteWhileOpen)
            assertFalse(db.isOpen())
            assertFalse(keyStore.isUnlocked())
            assertFalse(session.interruptedSaveNotice.value)

            // Re-unlock and simulate a timed-out flush during screen-off.
            assertEquals(VaultOutcome.Success, session.unlock(passphrase.copyOf()))
            val epoch2 = requireNotNull(session.currentUnlockEpoch())
            session.registerPendingFlush(epoch2) {
                delay(500L)
                true
            }

            session.onScreenOff()
            assertEquals(LockState.Locked, session.state.value)
            session.awaitTeardownForTest()
            assertFalse(db.isOpen())
            assertFalse(keyStore.isUnlocked())
            assertTrue(session.interruptedSaveNotice.value)
            assertFalse(session.isSessionEpochActive(epoch2))

            assertEquals(VaultOutcome.Success, session.unlock(passphrase.copyOf()))
            assertTrue(session.interruptedSaveNotice.value)
            session.acknowledgeInterruptedSave()
            assertFalse(session.interruptedSaveNotice.value)
        }

    private fun newSession(
        metadataStore: FakeMetadataStore = FakeMetadataStore(),
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        db: FakeDatabaseProvider = FakeDatabaseProvider(),
        keyStore: VaultKeyStore = VaultKeyStore(),
        biometric: FakeBiometricVaultKey = FakeBiometricVaultKey(),
        wipeMarkerStore: FakeWipeMarkerStore = FakeWipeMarkerStore(),
        elapsedRealtime: () -> Long = { 0L },
        externalFlowTimeoutMs: Long = 120_000L,
        pendingFlushTimeoutMs: Long = 1_500L,
        timerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ): VaultSession = VaultSession(
        metadataStore = metadataStore,
        settingsRepository = settings,
        databaseProvider = db,
        keyStore = keyStore,
        biometricVaultKey = biometric,
        wipeMarkerStore = wipeMarkerStore,
        elapsedRealtime = elapsedRealtime,
        externalFlowTimeoutMs = externalFlowTimeoutMs,
        pendingFlushTimeoutMs = pendingFlushTimeoutMs,
        timerDispatcher = timerDispatcher,
    )

    private class FakeMetadataStore : VaultMetadataStore {
        var vault: VaultMetadata? = null
        var biometric: BiometricMetadata? = null
        var nextLoadResult: VaultMetadataLoadResult? = null
        var loadException: Throwable? = null
        var failClearAll: Throwable? = null

        override suspend fun loadVaultMetadataState(): VaultMetadataLoadResult {
            loadException?.let { ex ->
                loadException = null
                throw ex
            }
            nextLoadResult?.let { result ->
                nextLoadResult = null
                return result
            }
            return vault?.let { VaultMetadataLoadResult.Valid(it) } ?: VaultMetadataLoadResult.Missing
        }

        override suspend fun saveVaultMetadataIfAbsent(metadata: VaultMetadata): Boolean {
            if (vault != null) return false
            vault = metadata
            return true
        }

        override suspend fun saveVaultMetadata(metadata: VaultMetadata) {
            vault = metadata
        }

        override suspend fun clearVaultMetadataIfMatches(metadata: VaultMetadata): Boolean {
            if (vault != metadata) return false
            vault = null
            return true
        }

        override suspend fun loadBiometricMetadata(): BiometricMetadata? = biometric

        override suspend fun saveBiometricMetadata(metadata: BiometricMetadata) {
            biometric = metadata
        }

        override suspend fun clearBiometricMetadata() {
            biometric = null
        }

        override suspend fun clearAll() {
            failClearAll?.let { throw it }
            vault = null
            biometric = null
        }
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val state = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = state

        override suspend fun current(): AppSettings = state.value

        override suspend fun setThemePreset(preset: ThemePreset) = Unit

        override suspend fun setDarkMode(mode: DarkMode) = Unit

        override suspend fun setAutoLock(interval: AutoLockInterval) {
            state.value = state.value.copy(autoLock = interval)
        }

        override suspend fun setSecureWindow(enabled: Boolean) = Unit

        override suspend fun setBiometricEnabled(enabled: Boolean) {
            state.value = state.value.copy(biometricEnabled = enabled)
        }
    }

    private class FakeDatabaseProvider : VaultDatabaseProvider {
        @Volatile
        private var open = false

        @Volatile
        var filesPresent = false

        @Volatile
        var failNextOpen: Throwable? = null

        @Volatile
        var lastDek: ByteArray? = null

        @Volatile
        private var enteredSignal: CompletableDeferred<Unit>? = null

        @Volatile
        private var releaseLatch: CountDownLatch? = null

        fun pauseNextOpen() {
            enteredSignal = CompletableDeferred()
            releaseLatch = CountDownLatch(1)
        }

        suspend fun awaitOpenEntered() {
            val signal = enteredSignal ?: error("pauseNextOpen() was not called")
            signal.await()
        }

        fun resumeOpen() {
            releaseLatch?.countDown()
        }

        override fun open(dek: ByteArray) {
            val entered = enteredSignal
            val release = releaseLatch
            if (entered != null && release != null) {
                enteredSignal = null
                entered.complete(Unit)
                try {
                    assertTrue("Timed out waiting to resume open", release.await(5, TimeUnit.SECONDS))
                } finally {
                    releaseLatch = null
                }
            }
            failNextOpen?.let { error ->
                failNextOpen = null
                throw error
            }
            lastDek = dek.copyOf()
            filesPresent = true
            open = true
        }

        override fun close() {
            open = false
        }

        override fun isOpen(): Boolean = open

        @Volatile
        var failDeleteDatabase = false

        @Volatile
        var failDeleteCache = false

        override fun hasDatabaseFiles(): Boolean = filesPresent

        override fun deleteDatabaseFiles(): Boolean {
            if (failDeleteDatabase) return false
            filesPresent = false
            return true
        }

        override fun deleteCache(): Boolean = !failDeleteCache
    }

    private class FakeBiometricVaultKey : BiometricVaultKey {
        companion object {
            const val ALIAS_V1 = "cairn.biometric.v1"
            const val ALIAS_V2 = "cairn.biometric.v2"
        }

        private val keys = mutableSetOf<String>()
        var activeAlias: String? = null
        var stagedAlias: String? = null
        var failDeleteAllKeys = false

        override fun isSupported(): Boolean = true

        override fun hasKey(alias: String): Boolean = alias in keys

        override fun prepareEnrollmentCipher(activeAlias: String?): EnrollmentCipher {
            val target = if (activeAlias == ALIAS_V1) ALIAS_V2 else ALIAS_V1
            keys.remove(target)
            keys.add(target)
            stagedAlias = target
            return EnrollmentCipher(target, newCipher())
        }

        override fun prepareDecryptCipher(alias: String, iv: ByteArray): Cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(ByteArray(32) { 7 }, "AES"),
                    GCMParameterSpec(128, iv),
                )
            }

        override fun wrapDek(cipher: Cipher, dek: ByteArray, alias: String): BiometricMetadata {
            activeAlias = alias
            cipher.updateAAD(CryptoAad.BIOMETRIC)
            val wrapped = cipher.doFinal(dek)
            return BiometricMetadata(alias = alias, iv = cipher.iv, wrappedDek = wrapped)
        }

        override fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray {
            cipher.updateAAD(CryptoAad.BIOMETRIC)
            return cipher.doFinal(metadata.wrappedDek)
        }

        override fun deleteKey(alias: String) {
            keys.remove(alias)
        }

        override fun deleteAllKeys(): Boolean {
            if (failDeleteAllKeys) return false
            keys.clear()
            return true
        }

        private fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(32) { 7 }, "AES"))
        }
    }

    private class FakeWipeMarkerStore : WipeMarkerStore {
        private var pending = false
        var failClear = false

        override fun isWipePending(): Boolean = pending

        override fun markWipeStarted() {
            pending = true
        }

        override fun clearWipeMarker(): Boolean {
            if (failClear) return false
            pending = false
            return true
        }
    }
}
