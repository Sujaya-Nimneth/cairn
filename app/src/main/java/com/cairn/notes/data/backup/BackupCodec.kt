package com.cairn.notes.data.backup

import com.cairn.notes.core.crypto.AesGcmCipher
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.DefaultSecureRandomSource
import com.cairn.notes.core.crypto.KeyDerivation
import com.cairn.notes.core.crypto.SecureRandomSource
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.AEADBadTagException

class BackupFormatException(message: String) : Exception(message)
class BackupDecryptionException(cause: Throwable) : Exception(cause)
class BackupVersionException(message: String) : Exception(message)

/**
 * Encrypted `.enc.json` envelope:
 *
 *   { format, version, kdf: { algorithm, iterations, salt }, cipher: { algorithm, iv }, ciphertext }
 *
 * The ciphertext is an AES-256-GCM blob (version ‖ IV ‖ ct ‖ tag) with AAD
 * `cairn:backup:v1`. The envelope's IV is validated against the blob on read.
 * Every export uses a fresh 32-byte salt and 96-bit IV.
 */
object BackupCodec {

    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_ITERATIONS = 5_000_000

    private const val CIPHER_ALGORITHM = "AES-256-GCM"
    private const val ENVELOPE_VERSION_V1 = 1

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encrypt(
        document: BackupDocument,
        passphrase: CharArray,
        random: SecureRandomSource = DefaultSecureRandomSource(),
        limits: BackupLimits = BackupLimits.STANDARD,
    ): String {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Backup passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val plaintext = encodePlaintext(document, limits).toByteArray(StandardCharsets.UTF_8)
        val salt = KeyDerivation.randomSalt(random)
        val iterations = KeyDerivation.DEFAULT_ITERATIONS
        val key = KeyDerivation.deriveKey(
            passphrase = passphrase,
            salt = salt,
            iterations = iterations,
        )
        return try {
            val blob = try {
                AesGcmCipher.encrypt(
                    key,
                    plaintext,
                    CryptoAad.backupV2(
                        kdfAlgorithm = KeyDerivation.ALGORITHM,
                        iterations = iterations,
                        salt = salt,
                        cipherAlgorithm = CIPHER_ALGORITHM,
                    ),
                    random,
                )
            } finally {
                plaintext.fill(0)
            }
            val iv = blob.copyOfRange(1, 1 + AesGcmCipher.IV_BYTES)
            val envelope = EncryptedBackupEnvelope(
                kdf = BackupKdf(
                    algorithm = KeyDerivation.ALGORITHM,
                    iterations = iterations,
                    salt = Base64.getEncoder().encodeToString(salt),
                ),
                cipher = BackupCipher(
                    algorithm = CIPHER_ALGORITHM,
                    iv = Base64.getEncoder().encodeToString(iv),
                ),
                ciphertext = Base64.getEncoder().encodeToString(blob),
            )
            val encoded = json.encodeToString(EncryptedBackupEnvelope.serializer(), envelope)
            if (encoded.toByteArray(StandardCharsets.UTF_8).size > limits.maxEncodedFileBytes) {
                throw BackupSizeLimitException("Encrypted backup exceeds maximum supported size")
            }
            encoded
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(
        envelopeJson: String,
        passphrase: CharArray,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): BackupDocument {
        if (envelopeJson.toByteArray(StandardCharsets.UTF_8).size > limits.maxEncodedFileBytes) {
            throw BackupSizeLimitException("Encrypted backup exceeds maximum supported size")
        }
        val envelope = try {
            json.decodeFromString(EncryptedBackupEnvelope.serializer(), envelopeJson)
        } catch (error: SerializationException) {
            throw BackupFormatException("Not a Cairn encrypted backup")
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("Malformed backup envelope")
        }

        if (envelope.format != EncryptedBackupEnvelope.FORMAT) {
            throw BackupFormatException("Unexpected backup format")
        }
        if (envelope.version != ENVELOPE_VERSION_V1 &&
            envelope.version != EncryptedBackupEnvelope.VERSION
        ) {
            throw BackupVersionException("Unsupported backup version ${envelope.version}")
        }
        if (envelope.kdf.algorithm != KeyDerivation.ALGORITHM) {
            throw BackupFormatException("Unsupported KDF")
        }
        if (envelope.kdf.iterations < KeyDerivation.DEFAULT_ITERATIONS) {
            throw BackupFormatException("KDF parameters are below the security floor")
        }
        if (envelope.kdf.iterations > MAX_ITERATIONS) {
            throw BackupFormatException("KDF parameters exceed the supported maximum")
        }
        if (envelope.cipher.algorithm != CIPHER_ALGORITHM) {
            throw BackupFormatException("Unsupported cipher")
        }

        val salt = try {
            Base64.getDecoder().decode(envelope.kdf.salt)
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("Invalid salt encoding")
        }
        val blob = try {
            Base64.getDecoder().decode(envelope.ciphertext)
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("Invalid ciphertext encoding")
        }
        val iv = try {
            Base64.getDecoder().decode(envelope.cipher.iv)
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("Invalid IV encoding")
        }
        if (salt.size != KeyDerivation.SALT_BYTES || iv.size != AesGcmCipher.IV_BYTES) {
            throw BackupFormatException("Invalid KDF or IV length")
        }
        if (blob.size <= 1 + AesGcmCipher.IV_BYTES + AesGcmCipher.TAG_BITS / 8) {
            throw BackupFormatException("Truncated ciphertext")
        }
        val blobIv = blob.copyOfRange(1, 1 + AesGcmCipher.IV_BYTES)
        if (!blobIv.contentEquals(iv)) {
            throw BackupFormatException("Envelope IV does not match ciphertext")
        }

        val key = KeyDerivation.deriveKey(
            passphrase = passphrase,
            salt = salt,
            iterations = envelope.kdf.iterations,
        )
        return try {
            val aad = if (envelope.version == ENVELOPE_VERSION_V1) {
                CryptoAad.BACKUP
            } else {
                CryptoAad.backupV2(
                    kdfAlgorithm = envelope.kdf.algorithm,
                    iterations = envelope.kdf.iterations,
                    salt = salt,
                    cipherAlgorithm = envelope.cipher.algorithm,
                )
            }
            val plaintext = try {
                AesGcmCipher.decrypt(key, blob, aad)
            } catch (error: AEADBadTagException) {
                throw BackupDecryptionException(error)
            } catch (error: IllegalArgumentException) {
                throw BackupFormatException("Malformed ciphertext")
            }
            try {
                if (plaintext.size > limits.maxPlaintextJsonBytes) {
                    throw BackupSizeLimitException("Decrypted backup exceeds maximum supported size")
                }
                val document = json.decodeFromString(
                    BackupDocument.serializer(),
                    plaintext.toString(StandardCharsets.UTF_8),
                )
                if (document.format != BackupDocument.FORMAT) {
                    throw BackupFormatException("Unexpected document format")
                }
                if (document.version > BackupDocument.VERSION) {
                    throw BackupVersionException("Unsupported document version ${document.version}")
                }
                BackupValidator.validateDocument(document, limits)
                document
            } catch (error: BackupSizeLimitException) {
                throw error
            } catch (error: BackupFormatException) {
                throw error
            } catch (error: BackupVersionException) {
                throw error
            } catch (error: SerializationException) {
                throw BackupFormatException("Backup content is not a Cairn document")
            } catch (error: IllegalArgumentException) {
                throw BackupFormatException("Malformed backup content")
            } finally {
                plaintext.fill(0)
            }
        } finally {
            key.fill(0)
        }
    }

    fun decodePlaintext(
        jsonText: String,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): BackupDocument {
        if (jsonText.toByteArray(StandardCharsets.UTF_8).size > limits.maxPlaintextJsonBytes) {
            throw BackupSizeLimitException("JSON backup exceeds maximum supported size")
        }
        val document = try {
            json.decodeFromString(BackupDocument.serializer(), jsonText)
        } catch (error: SerializationException) {
            throw BackupFormatException("Not a Cairn JSON backup")
        } catch (error: IllegalArgumentException) {
            throw BackupFormatException("Malformed JSON backup")
        }
        if (document.format != BackupDocument.FORMAT) {
            throw BackupFormatException("Unexpected document format")
        }
        if (document.version > BackupDocument.VERSION) {
            throw BackupVersionException("Unsupported document version ${document.version}")
        }
        BackupValidator.validateDocument(document, limits)
        return document
    }

    fun encodePlaintext(
        document: BackupDocument,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): String {
        BackupValidator.validateDocument(document, limits)
        val encoded = json.encodeToString(
            BackupDocument.serializer(),
            document.copy(format = BackupDocument.FORMAT, version = BackupDocument.VERSION),
        )
        if (encoded.toByteArray(StandardCharsets.UTF_8).size > limits.maxPlaintextJsonBytes) {
            throw BackupSizeLimitException("Backup JSON exceeds maximum supported size")
        }
        return encoded
    }

    fun looksEncrypted(text: String): Boolean =
        Regex("\"format\"\\s*:\\s*\"${EncryptedBackupEnvelope.FORMAT}\"").containsMatchIn(text)
}
