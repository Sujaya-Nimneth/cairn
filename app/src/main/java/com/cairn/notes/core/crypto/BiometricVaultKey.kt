package com.cairn.notes.core.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import com.cairn.notes.domain.model.BiometricMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject

/** A freshly generated enrollment key and the cipher authorized by BiometricPrompt. */
data class EnrollmentCipher(
    val alias: String,
    val cipher: Cipher,
)

/**
 * Android Keystore wrapper used for biometric unlock.
 *
 * The Keystore key requires user authentication for every operation
 * (auth-per-use). `BiometricPrompt` receives the prepared [Cipher] in a
 * `CryptoObject`; only after `onAuthenticationSucceeded` may `doFinal` run.
 */
interface BiometricVaultKey {
    fun isSupported(): Boolean
    fun hasKey(alias: String): Boolean

    /**
     * Creates a key under the inactive alias so an existing enrollment keeps
     * working until the new one is successfully wrapped and persisted.
     */
    fun prepareEnrollmentCipher(activeAlias: String?): EnrollmentCipher
    fun prepareDecryptCipher(alias: String, iv: ByteArray): Cipher
    fun wrapDek(cipher: Cipher, dek: ByteArray, alias: String): BiometricMetadata
    fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray
    fun deleteKey(alias: String)
    fun deleteAllKeys(): Boolean
}

class AndroidBiometricVaultKey @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : BiometricVaultKey {

    companion object {
        const val ALIAS_V1 = "cairn.biometric.v1"
        const val ALIAS_V2 = "cairn.biometric.v2"
        private val KNOWN_ALIASES = setOf(ALIAS_V1, ALIAS_V2)
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128

        fun canAuthenticate(context: Context): Boolean =
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG,
            ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private val keyStore: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override fun isSupported(): Boolean = canAuthenticate(context)

    override fun hasKey(alias: String): Boolean =
        alias in KNOWN_ALIASES && keyStore.containsAlias(alias)

    override fun prepareEnrollmentCipher(activeAlias: String?): EnrollmentCipher {
        // Toggle aliases so the live key is never deleted before the new
        // enrollment succeeds. With no active alias, V1 is the staging slot.
        val target = if (activeAlias == ALIAS_V1) ALIAS_V2 else ALIAS_V1
        createKey(target)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, secretKey(target))
        }
        return EnrollmentCipher(alias = target, cipher = cipher)
    }

    override fun prepareDecryptCipher(alias: String, iv: ByteArray): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
            init(
                Cipher.DECRYPT_MODE,
                secretKey(alias),
                GCMParameterSpec(TAG_BITS, iv),
            )
        }

    /**
     * Runs after the biometric prompt authorizes [cipher]. AAD is applied
     * post-authentication so no operation touches the key before the prompt.
     */
    override fun wrapDek(cipher: Cipher, dek: ByteArray, alias: String): BiometricMetadata {
        require(alias in KNOWN_ALIASES) { "Unknown biometric key alias" }
        cipher.updateAAD(CryptoAad.BIOMETRIC)
        val wrapped = cipher.doFinal(dek)
        return BiometricMetadata(
            alias = alias,
            iv = cipher.iv,
            wrappedDek = wrapped,
        )
    }

    /** Runs after the biometric prompt authorizes [cipher]. */
    override fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray {
        require(metadata.alias in KNOWN_ALIASES) { "Unknown biometric key alias" }
        cipher.updateAAD(CryptoAad.BIOMETRIC)
        val dek = cipher.doFinal(metadata.wrappedDek)
        require(dek.size == AesGcmCipher.KEY_BYTES) { "Invalid biometric-wrapped key" }
        return dek
    }

    override fun deleteKey(alias: String) {
        if (alias in KNOWN_ALIASES && keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    override fun deleteAllKeys(): Boolean {
        var allDeleted = true
        KNOWN_ALIASES.forEach { alias ->
            try {
                if (keyStore.containsAlias(alias)) {
                    keyStore.deleteEntry(alias)
                }
                if (keyStore.containsAlias(alias)) {
                    allDeleted = false
                }
            } catch (_: Throwable) {
                allDeleted = false
            }
        }
        return allDeleted
    }

    private fun createKey(alias: String) {
        deleteKey(alias)
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG,
            )
        }

        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(builder.build())
            generateKey()
        }
    }

    private fun secretKey(alias: String): SecretKey {
        require(alias in KNOWN_ALIASES) { "Unknown biometric key alias" }
        return (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
            ?: error("Biometric key is missing")
    }
}
