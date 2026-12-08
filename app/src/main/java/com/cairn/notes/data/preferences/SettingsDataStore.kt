package com.cairn.notes.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

val Context.cairnDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cairn_prefs",
)

@Singleton
class SettingsDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository, VaultMetadataStore {

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) emit(emptyPreferences()) else throw throwable
        }
        .map { it.toAppSettings() }

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun setThemePreset(preset: ThemePreset) {
        dataStore.edit { it[Keys.THEME_PRESET] = preset.name }
    }

    override suspend fun setDarkMode(mode: DarkMode) {
        dataStore.edit { it[Keys.DARK_MODE] = mode.name }
    }

    override suspend fun setAutoLock(interval: AutoLockInterval) {
        dataStore.edit { it[Keys.AUTO_LOCK_MINUTES] = interval.minutes }
    }

    override suspend fun setSecureWindow(enabled: Boolean) {
        dataStore.edit { it[Keys.SECURE_WINDOW] = enabled }
    }

    override suspend fun setBiometricEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    override suspend fun loadVaultMetadata(): VaultMetadata? {
        val prefs = dataStore.data.first()
        val salt = prefs[Keys.VAULT_SALT]?.decode() ?: return null
        val wrapped = prefs[Keys.VAULT_WRAPPED_DEK]?.decode() ?: return null
        val iterations = prefs[Keys.VAULT_ITERATIONS] ?: return null
        val version = prefs[Keys.VAULT_VERSION] ?: return null
        val kdf = prefs[Keys.VAULT_KDF] ?: return null
        val createdAt = prefs[Keys.VAULT_CREATED_AT] ?: 0L
        return VaultMetadata(
            version = version,
            kdfAlgorithm = kdf,
            iterations = iterations,
            salt = salt,
            wrappedDek = wrapped,
            createdAt = createdAt,
        )
    }

    override suspend fun saveVaultMetadata(metadata: VaultMetadata) {
        dataStore.edit { prefs ->
            prefs[Keys.VAULT_VERSION] = metadata.version
            prefs[Keys.VAULT_KDF] = metadata.kdfAlgorithm
            prefs[Keys.VAULT_ITERATIONS] = metadata.iterations
            prefs[Keys.VAULT_SALT] = metadata.salt.encode()
            prefs[Keys.VAULT_WRAPPED_DEK] = metadata.wrappedDek.encode()
            prefs[Keys.VAULT_CREATED_AT] = metadata.createdAt
        }
    }

    override suspend fun loadBiometricMetadata(): BiometricMetadata? {
        val prefs = dataStore.data.first()
        val alias = prefs[Keys.BIOMETRIC_ALIAS] ?: return null
        val iv = prefs[Keys.BIOMETRIC_IV]?.decode() ?: return null
        val wrapped = prefs[Keys.BIOMETRIC_WRAPPED_DEK]?.decode() ?: return null
        return BiometricMetadata(alias = alias, iv = iv, wrappedDek = wrapped)
    }

    override suspend fun saveBiometricMetadata(metadata: BiometricMetadata) {
        dataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ALIAS] = metadata.alias
            prefs[Keys.BIOMETRIC_IV] = metadata.iv.encode()
            prefs[Keys.BIOMETRIC_WRAPPED_DEK] = metadata.wrappedDek.encode()
            prefs[Keys.BIOMETRIC_ENABLED] = true
        }
    }

    override suspend fun clearBiometricMetadata() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.BIOMETRIC_ALIAS)
            prefs.remove(Keys.BIOMETRIC_IV)
            prefs.remove(Keys.BIOMETRIC_WRAPPED_DEK)
            prefs[Keys.BIOMETRIC_ENABLED] = false
        }
    }

    override suspend fun clearAll() {
        dataStore.edit { it.clear() }
    }

    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        themePreset = this[Keys.THEME_PRESET]
            ?.let { runCatching { ThemePreset.valueOf(it) }.getOrNull() }
            ?: ThemePreset.NEUTRAL,
        darkMode = this[Keys.DARK_MODE]
            ?.let { runCatching { DarkMode.valueOf(it) }.getOrNull() }
            ?: DarkMode.SYSTEM,
        autoLock = AutoLockInterval.fromMinutes(
            this[Keys.AUTO_LOCK_MINUTES] ?: AutoLockInterval.IMMEDIATELY.minutes,
        ),
        secureWindow = this[Keys.SECURE_WINDOW] ?: true,
        biometricEnabled = this[Keys.BIOMETRIC_ENABLED] ?: false,
    )

    private object Keys {
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val DARK_MODE = stringPreferencesKey("dark_mode")
        val AUTO_LOCK_MINUTES = longPreferencesKey("auto_lock_minutes")
        val SECURE_WINDOW = booleanPreferencesKey("secure_window")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")

        val VAULT_VERSION = intPreferencesKey("vault_version")
        val VAULT_KDF = stringPreferencesKey("vault_kdf")
        val VAULT_ITERATIONS = intPreferencesKey("vault_iterations")
        val VAULT_SALT = stringPreferencesKey("vault_salt")
        val VAULT_WRAPPED_DEK = stringPreferencesKey("vault_wrapped_dek")
        val VAULT_CREATED_AT = longPreferencesKey("vault_created_at")

        val BIOMETRIC_ALIAS = stringPreferencesKey("biometric_alias")
        val BIOMETRIC_IV = stringPreferencesKey("biometric_iv")
        val BIOMETRIC_WRAPPED_DEK = stringPreferencesKey("biometric_wrapped_dek")
    }
}

private fun ByteArray.encode(): String = Base64.getEncoder().encodeToString(this)
private fun String.decode(): ByteArray = Base64.getDecoder().decode(this)
