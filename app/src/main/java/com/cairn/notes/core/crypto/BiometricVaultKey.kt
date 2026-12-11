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

/**
 * Android Keystore wrapper used for biometric unlock.
 *
 * The Keystore key requires user authentication for every operation
 * (auth-per-use). `BiometricPrompt` receives the prepared [Cipher] in a
 * `CryptoObject`; only after `onAuthenticationSucceeded` may `doFinal` run.
 */
interface BiometricVaultKey {
    fun isSupported(): Boolean
    fun hasKey(): Boolean
    fun createKey()
    fun deleteKey()
    fun prepareEncryptCipher(): Cipher
    fun prepareDecryptCipher(iv: ByteArray): Cipher
    fun wrapDek(cipher: Cipher, dek: ByteArray): BiometricMetadata
    fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray
}

class AndroidBiometricVaultKey @Inject constructor(
    @ApplicationContext private val context: Context,
) : BiometricVaultKey {

    companion object {
        const val ALIAS = "cairn.biometric.v1"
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

    override fun hasKey(): Boolean = keyStore.containsAlias(ALIAS)

    override fun createKey() {
        deleteKey()
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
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

    override fun deleteKey() {
        if (keyStore.containsAlias(ALIAS)) {
            keyStore.deleteEntry(ALIAS)
        }
    }

    override fun prepareEncryptCipher(): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, secretKey())
        }

    override fun prepareDecryptCipher(iv: ByteArray): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
            init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(TAG_BITS, iv),
            )
        }

    /**
     * Runs after the biometric prompt authorizes [cipher]. AAD is applied
     * post-authentication so no operation touches the key before the prompt.
     */
    override fun wrapDek(cipher: Cipher, dek: ByteArray): BiometricMetadata {
        cipher.updateAAD(CryptoAad.BIOMETRIC)
        val wrapped = cipher.doFinal(dek)
        return BiometricMetadata(
            alias = ALIAS,
            iv = cipher.iv,
            wrappedDek = wrapped,
        )
    }

    /** Runs after the biometric prompt authorizes [cipher]. */
    override fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata): ByteArray {
        cipher.updateAAD(CryptoAad.BIOMETRIC)
        val dek = cipher.doFinal(metadata.wrappedDek)
        require(dek.size == AesGcmCipher.KEY_BYTES) { "Invalid biometric-wrapped key" }
        return dek
    }

    private fun secretKey(): SecretKey =
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            ?: error("Biometric key is missing")
}
