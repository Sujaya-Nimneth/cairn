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
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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

    private fun newSession(
        metadataStore: FakeMetadataStore = FakeMetadataStore(),
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        db: FakeDatabaseProvider = FakeDatabaseProvider(),
        keyStore: VaultKeyStore = VaultKeyStore(),
        biometric: FakeBiometricVaultKey = FakeBiometricVaultKey(),
    ): VaultSession = VaultSession(
        metadataStore = metadataStore,
        settingsRepository = settings,
        databaseProvider = db,
        keyStore = keyStore,
        biometricVaultKey = biometric,
    )

    private class FakeMetadataStore : VaultMetadataStore {
        var vault: VaultMetadata? = null
        var biometric: BiometricMetadata? = null

        override suspend fun loadVaultMetadata(): VaultMetadata? = vault

        override suspend fun saveVaultMetadata(metadata: VaultMetadata) {
            vault = metadata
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
        var lastDek: ByteArray? = null

        override fun open(dek: ByteArray) {
            lastDek = dek.copyOf()
            open = true
        }

        override fun close() {
            open = false
        }

        override fun isOpen(): Boolean = open

        override fun deleteDatabaseFiles() = Unit

        override fun deleteCache() = Unit
    }

    private class FakeBiometricVaultKey : BiometricVaultKey {
        companion object {
            const val ALIAS_V1 = "cairn.biometric.v1"
            const val ALIAS_V2 = "cairn.biometric.v2"
        }

        private val keys = mutableSetOf<String>()
        var activeAlias: String? = null
        var stagedAlias: String? = null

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

        override fun deleteAllKeys() {
            keys.clear()
        }

        private fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(32) { 7 }, "AES"))
        }
    }
}
