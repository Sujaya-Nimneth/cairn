package com.cairn.notes.ui.vault

import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.EnrollmentCipher
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.core.session.LockState
import com.cairn.notes.core.session.VaultDatabaseProvider
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.core.session.WipeMarkerStore
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.model.VaultMetadataLoadResult
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val passphrase = "correct horse battery staple"

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `password create and unlock reset passphrase confirmation and visibility`() =
        runTest(dispatcher.scheduler) {
            val session = newSession()
            session.initialize()
            val viewModel = VaultViewModel(session)
            advanceUntilIdle()

            assertTrue(viewModel.state.value.isCreating)
            viewModel.onPassphraseChange(passphrase)
            viewModel.onConfirmationChange(passphrase)
            viewModel.togglePassphraseVisibility()
            assertTrue(viewModel.state.value.showPassphrase)

            viewModel.submit()
            advanceUntilIdle()

            assertEquals(LockState.Unlocked, session.state.value)
            assertEquals("", viewModel.state.value.passphrase)
            assertEquals("", viewModel.state.value.confirmation)
            assertFalse(viewModel.state.value.showPassphrase)
            assertNull(viewModel.state.value.error)

            session.lock()
            session.awaitTeardownForTest()
            advanceUntilIdle()

            assertFalse(viewModel.state.value.isCreating)
            assertEquals("", viewModel.state.value.passphrase)
            assertFalse(viewModel.state.value.showPassphrase)
        }

    @Test
    fun `biometric unlock clears typed passphrase and visibility`() =
        runTest(dispatcher.scheduler) {
            val session = newSession()
            session.initialize()
            session.createVault(passphrase.toCharArray())
            val enroll = requireNotNull(session.prepareBiometricEnrollmentCipher())
            assertTrue(session.enableBiometric(enroll))
            session.lock()
            session.awaitTeardownForTest()

            val viewModel = VaultViewModel(session)
            advanceUntilIdle()

            viewModel.onPassphraseChange("partial-input")
            viewModel.togglePassphraseVisibility()
            val bioCipher = requireNotNull(viewModel.prepareBiometricCipher())
            viewModel.onBiometricSuccess(bioCipher)
            advanceUntilIdle()

            assertEquals(LockState.Unlocked, session.state.value)
            assertEquals("", viewModel.state.value.passphrase)
            assertEquals("", viewModel.state.value.confirmation)
            assertFalse(viewModel.state.value.showPassphrase)
            assertNull(viewModel.state.value.error)

            // Locking again returns to empty and masked state even if error was shown before.
            session.lock()
            session.awaitTeardownForTest()
            advanceUntilIdle()
            assertEquals("", viewModel.state.value.passphrase)
            assertFalse(viewModel.state.value.showPassphrase)
            assertNull(viewModel.state.value.error)
        }

    private fun newSession(): VaultSession = VaultSession(
        metadataStore = InMemoryMetadataStore(),
        settingsRepository = InMemorySettingsRepository(),
        databaseProvider = InMemoryDatabaseProvider(),
        keyStore = VaultKeyStore(),
        biometricVaultKey = InMemoryBiometricKey(),
        wipeMarkerStore = InMemoryWipeMarkerStore(),
        elapsedRealtime = { 0L },
        ioDispatcher = dispatcher,
        timerDispatcher = dispatcher,
        defaultDispatcher = dispatcher,
    )

    private class InMemoryWipeMarkerStore : WipeMarkerStore {
        private var pending = false
        override fun isWipePending(): Boolean = pending
        override fun markWipeStarted() {
            pending = true
        }

        override fun clearWipeMarker(): Boolean {
            pending = false
            return true
        }
    }

    private class InMemoryMetadataStore : VaultMetadataStore {
        private var vault: VaultMetadata? = null
        private var biometric: BiometricMetadata? = null

        override suspend fun loadVaultMetadataState(): VaultMetadataLoadResult =
            vault?.let { VaultMetadataLoadResult.Valid(it) } ?: VaultMetadataLoadResult.Missing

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
            vault = null
            biometric = null
        }
    }

    private class InMemorySettingsRepository : SettingsRepository {
        private val flow = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = flow
        override suspend fun current(): AppSettings = flow.value
        override suspend fun setThemePreset(preset: ThemePreset) = Unit
        override suspend fun setDarkMode(mode: DarkMode) = Unit
        override suspend fun setAutoLock(interval: AutoLockInterval) = Unit
        override suspend fun setSecureWindow(enabled: Boolean) = Unit
        override suspend fun setBiometricEnabled(enabled: Boolean) = Unit
    }

    private class InMemoryDatabaseProvider : VaultDatabaseProvider {
        private var open = false
        private var files = false
        override fun open(dek: ByteArray) {
            open = true
            files = true
        }

        override fun close() {
            open = false
        }

        override fun isOpen(): Boolean = open
        override fun hasDatabaseFiles(): Boolean = files
        override fun deleteDatabaseFiles(): Boolean {
            files = false
            return true
        }

        override fun deleteCache(): Boolean = true
    }

    private class InMemoryBiometricKey : BiometricVaultKey {
        private val keys = mutableSetOf<String>()
        override fun isSupported(): Boolean = true
        override fun hasKey(alias: String): Boolean = alias in keys
        override fun prepareEnrollmentCipher(activeAlias: String?): EnrollmentCipher {
            val alias = if (activeAlias == "cairn.biometric.v1") "cairn.biometric.v2" else "cairn.biometric.v1"
            keys.add(alias)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(32) { 5 }, "AES"))
            }
            return EnrollmentCipher(alias, cipher)
        }

        override fun prepareDecryptCipher(alias: String, iv: ByteArray): Cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(ByteArray(32) { 5 }, "AES"),
                    GCMParameterSpec(128, iv),
                )
            }

        override fun wrapDek(cipher: Cipher, dek: ByteArray, alias: String): BiometricMetadata {
            cipher.updateAAD(CryptoAad.BIOMETRIC)
            return BiometricMetadata(alias, cipher.iv, cipher.doFinal(dek))
        }

        override fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray {
            cipher.updateAAD(CryptoAad.BIOMETRIC)
            return cipher.doFinal(metadata.wrappedDek)
        }

        override fun deleteKey(alias: String) {
            keys.remove(alias)
        }

        override fun deleteAllKeys(): Boolean {
            keys.clear()
            return true
        }
    }
}
